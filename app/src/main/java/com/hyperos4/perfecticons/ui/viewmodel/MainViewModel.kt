package com.hyperos4.perfecticons.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.ChangelogEntry
import com.hyperos4.perfecticons.data.model.DynamicAppItem
import com.hyperos4.perfecticons.data.model.HighlightLayerPolicy
import com.hyperos4.perfecticons.data.model.HighlightParams
import com.hyperos4.perfecticons.data.model.HyperOs4MaskProfile
import com.hyperos4.perfecticons.data.model.HyperOs4StylePreset
import com.hyperos4.perfecticons.data.model.LocalCacheIndex
import com.hyperos4.perfecticons.data.model.MirrorPreset
import com.hyperos4.perfecticons.data.model.OutputFormat
import com.hyperos4.perfecticons.data.network.GitHubIconRepository
import com.hyperos4.perfecticons.data.prefs.AppPreferences
import com.hyperos4.perfecticons.domain.system.HyperOs4Detector
import com.hyperos4.perfecticons.domain.system.HyperOs4Environment
import com.hyperos4.perfecticons.service.BuildForegroundService
import com.hyperos4.perfecticons.service.BuildProgressBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)
    private val repo = GitHubIconRepository(application.cacheDir)

    val environment: HyperOs4Environment = HyperOs4Detector.detect()
    val progress = BuildProgressBus.progress

    val config: StateFlow<BuildConfigState> = prefs.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BuildConfigState(),
    )

    private val _cacheIndex = MutableStateFlow(prefs.loadCacheIndex())
    val cacheIndex: StateFlow<LocalCacheIndex> = _cacheIndex.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(prefs.calculateCacheSizeBytes(application.cacheDir))
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _dynamicApps = MutableStateFlow<List<DynamicAppItem>>(emptyList())
    val dynamicApps: StateFlow<List<DynamicAppItem>> = _dynamicApps.asStateFlow()

    private val _changelogEntries = MutableStateFlow<List<ChangelogEntry>>(emptyList())
    val changelogEntries: StateFlow<List<ChangelogEntry>> = _changelogEntries.asStateFlow()

    private val _changelogStatus = MutableStateFlow("点击“刷新提交记录”拉取上游图标仓库最新更新历史。")
    val changelogStatus: StateFlow<String> = _changelogStatus.asStateFlow()

    private var lastRequestedFormat: OutputFormat = OutputFormat.MTZ

    init {
        refreshDynamicAppsList()
    }

    fun selectStylePreset(preset: HyperOs4StylePreset) {
        viewModelScope.launch {
            prefs.updateConfig {
                it.copy(
                    stylePreset = preset,
                    highlightPolicy = preset.defaultHighlightPolicy,
                )
            }
            refreshDynamicAppsList()
        }
    }

    fun selectMaskProfile(maskProfile: HyperOs4MaskProfile) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(maskProfile = maskProfile) }
        }
    }

    fun selectHighlightPolicy(policy: HighlightLayerPolicy) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(highlightPolicy = policy) }
        }
    }

    fun updateHighlightParams(transform: (HighlightParams) -> HighlightParams) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(highlightParams = transform(it.highlightParams)) }
        }
    }

    fun setDisableAllDynamicIcons(disable: Boolean) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(disableAllDynamicIcons = disable) }
        }
    }

    fun setRestoreClassicSystemDynamicIcons(enabled: Boolean) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(restoreClassicSystemDynamicIcons = enabled) }
            refreshDynamicAppsList()
        }
    }

    fun toggleDisabledDynamicPackage(pkg: String) {
        viewModelScope.launch {
            prefs.updateConfig { current ->
                val next = current.disabledDynamicPackages.toMutableSet()
                if (!next.add(pkg)) next.remove(pkg)
                current.copy(disabledDynamicPackages = next)
            }
        }
    }

    fun clearDisabledDynamicPackages() {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(disabledDynamicPackages = emptySet()) }
        }
    }

    fun setCustomIconsUri(uriString: String?) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(customIconsTreeUri = uriString) }
        }
    }

    fun setOutputDirUri(uriString: String?) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(outputDirTreeUri = uriString) }
        }
    }

    fun updateNetworkSettings(
        concurrency: Int,
        token: String,
        mirrorPreset: MirrorPreset,
        rawMirrorPrefix: String,
        apiMirrorPrefix: String,
    ) {
        viewModelScope.launch {
            prefs.updateConfig {
                it.copy(
                    downloadConcurrency = concurrency.coerceIn(2, 8),
                    githubToken = token.trim(),
                    mirrorPreset = mirrorPreset,
                    rawMirrorPrefix = rawMirrorPrefix.trim(),
                    apiMirrorPrefix = apiMirrorPrefix.trim(),
                )
            }
        }
    }

    fun setMountProductPath(enabled: Boolean) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(mountProductPartitionPath = enabled) }
        }
    }

    fun setBlockMarketIconOverride(enabled: Boolean) {
        viewModelScope.launch {
            prefs.updateConfig { it.copy(blockMarketIconOverride = enabled) }
        }
    }

    fun startBuild(format: OutputFormat, useCacheOnly: Boolean = false) {
        lastRequestedFormat = format
        BuildForegroundService.startBuild(getApplication(), format, useCacheOnly)
    }

    fun retryWithCacheFallback() {
        startBuild(lastRequestedFormat, useCacheOnly = true)
    }

    fun cancelBuild() {
        BuildForegroundService.cancelBuild(getApplication())
    }

    fun refreshCacheStats() {
        _cacheIndex.value = prefs.loadCacheIndex()
        _cacheSizeBytes.value = prefs.calculateCacheSizeBytes(getApplication<Application>().cacheDir)
        refreshDynamicAppsList()
    }

    fun refreshDynamicAppsList() {
        viewModelScope.launch {
            val cfg = prefs.getConfig()
            val idx = prefs.loadCacheIndex()
            _dynamicApps.value = repo.listCachedDynamicApps(cfg, idx)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            prefs.clearIconCache(getApplication<Application>().cacheDir)
            refreshCacheStats()
        }
    }

    fun refreshChangelog() {
        viewModelScope.launch {
            _changelogStatus.value = "正在从上游仓库拉取最新提交记录…"
            val entries = repo.fetchChangelogEntries(prefs.getConfig())
            _changelogEntries.value = entries
            _changelogStatus.value = if (entries.isEmpty()) {
                "暂时无法拉取更新记录，请检查网络或在设置中切换 GitHub 镜像。"
            } else {
                "已同步最近 ${entries.size} 条图标仓库更新记录"
            }
            refreshCacheStats()
        }
    }
}
