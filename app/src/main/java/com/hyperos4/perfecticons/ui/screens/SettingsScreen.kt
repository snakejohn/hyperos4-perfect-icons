package com.hyperos4.perfecticons.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperos4.perfecticons.data.model.MirrorPreset
import com.hyperos4.perfecticons.ui.theme.SoftGlassCard
import com.hyperos4.perfecticons.ui.viewmodel.MainViewModel

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onPickOutputDir: () -> Unit,
    onResetOutputDir: () -> Unit,
) {
    val config by viewModel.config.collectAsState()
    val cacheBytes by viewModel.cacheSizeBytes.collectAsState()

    var concurrency by remember(config.downloadConcurrency) { mutableFloatStateOf(config.downloadConcurrency.toFloat()) }
    var tokenText by remember(config.githubToken) { mutableStateOf(config.githubToken) }
    var selectedMirror by remember(config.mirrorPreset) { mutableStateOf(config.mirrorPreset) }
    var rawMirrorText by remember(config.rawMirrorPrefix) { mutableStateOf(config.rawMirrorPrefix) }
    var apiMirrorText by remember(config.apiMirrorPrefix) { mutableStateOf(config.apiMirrorPrefix) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("输出与澎湃OS 4 模块挂载", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("产物输出目录（SAF）", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (config.outputDirTreeUri.isNullOrBlank()) "默认：Download/HyperOS4PerfectIcons" else "已指定自定义 SAF 目录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!config.outputDirTreeUri.isNullOrBlank()) {
                            TextButton(onClick = onResetOutputDir) { Text("重置") }
                        }
                        OutlinedButton(onClick = onPickOutputDir) { Text("更改") }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("优先挂载 /product/media 主题分区", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "对齐澎湃OS 4 MiuiHome (libapp.so) 硬编码路径与 KernelSU OverlayFS",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.mountProductPartitionPath,
                        onCheckedChange = { viewModel.setMountProductPath(it) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("拦截小米应用商店云端图标覆盖", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "锁定 download_icon、cache/icons 与澎湃OS 4 新增的 files/miui_mod_icons",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.blockMarketIconOverride,
                        onCheckedChange = { viewModel.setBlockMarketIconOverride(it) },
                    )
                }
            }
        }

        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GitHub 同步与镜像加速", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("下载并发数：${concurrency.toInt()} 协程", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = concurrency,
                    onValueChange = { concurrency = it },
                    valueRange = 2f..8f,
                    steps = 5,
                )

                Text("镜像通道选择", style = MaterialTheme.typography.labelLarge)
                MirrorPreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMirror = preset }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedMirror == preset,
                            onClick = { selectedMirror = preset },
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(preset.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (selectedMirror == MirrorPreset.CUSTOM) {
                    OutlinedTextField(
                        value = rawMirrorText,
                        onValueChange = { rawMirrorText = it },
                        label = { Text("自定义 Raw 镜像前缀（支持代理前缀或 jsDelivr @ 结尾）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apiMirrorText,
                        onValueChange = { apiMirrorText = it },
                        label = { Text("自定义 API 镜像前缀（可选，留空走官方 API）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedTextField(
                    value = tokenText,
                    onValueChange = { tokenText = it },
                    label = { Text("GitHub Personal Access Token（仅发送至官方域名，绝不发往镜像）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = {
                        viewModel.updateNetworkSettings(
                            concurrency = concurrency.toInt(),
                            token = tokenText,
                            mirrorPreset = selectedMirror,
                            rawMirrorPrefix = rawMirrorText,
                            apiMirrorPrefix = apiMirrorText,
                        )
                    },
                ) {
                    Text("保存网络设置")
                }
            }
        }

        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("缓存管理", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val sizeMb = cacheBytes / (1024.0 * 1024.0)
                Text("当前图标缓存占用：%.2f MB（支持多主题共存免重复下载）".format(sizeMb), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { viewModel.clearCache() }) {
                    Text("一键清理图标缓存")
                }
            }
        }
    }
}
