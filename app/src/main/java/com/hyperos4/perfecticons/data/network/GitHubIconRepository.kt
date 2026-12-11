package com.hyperos4.perfecticons.data.network

import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.ChangelogEntry
import com.hyperos4.perfecticons.data.model.DynamicAppItem
import com.hyperos4.perfecticons.data.model.GitHubTreeEntry
import com.hyperos4.perfecticons.data.model.LocalCacheIndex
import com.hyperos4.perfecticons.data.model.MirrorPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.xml.parsers.DocumentBuilderFactory

class RateLimitException(message: String) : IOException(message)

@Serializable
private data class GitHubCommitResponse(
    val sha: String,
    val commit: CommitInner,
) {
    @Serializable
    data class CommitInner(
        val message: String = "",
        val author: AuthorInner = AuthorInner(),
        val committer: Committer = Committer(),
    )

    @Serializable
    data class AuthorInner(val name: String = "", val date: String = "")

    @Serializable
    data class Committer(val name: String = "", val date: String = "")
}

@Serializable
private data class GitHubTreeResponse(
    val sha: String,
    val tree: List<GitHubTreeEntry>,
    val truncated: Boolean = false,
)

data class SyncDiffPlan(
    val targetCommitSha: String,
    val targetCommitDate: String,
    val etag: String,
    val activePrefixes: List<String>,
    val toDownload: List<GitHubTreeEntry>,
    val toDelete: List<String>,
    val mergedEntries: Map<String, String>,
    val adaptedIconCount: Int,
    val dynamicPackages: List<String>,
)

/**
 * 仓库路径合法性与按主题范围过滤规则（防御路径穿越与空字符注入）
 */
object RepositoryPathRules {
    const val CLASSIC_SYSTEM_DYNAMIC_PREFIX = "themes/Hyper/layer_animating_icons/"

    fun isValidRepoPath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith('/') || path.contains('\\') || '\u0000' in path) return false
        return path.split('/').all { seg -> seg.isNotEmpty() && seg != "." && seg != ".." }
    }

    fun requiredPrefixes(
        repoThemeId: String?,
        restoreClassicSystemDynamicIcons: Boolean = false,
    ): List<String> = buildList {
        add("icons/")
        if (!repoThemeId.isNullOrBlank()) {
            require(repoThemeId.matches(Regex("[A-Za-z0-9_-]+"))) { "非法的主题目录名: $repoThemeId" }
            add("themes/$repoThemeId/")
        }
        if (restoreClassicSystemDynamicIcons && repoThemeId != "Hyper") {
            add(CLASSIC_SYSTEM_DYNAMIC_PREFIX)
        }
        add("themes/common/")
        add("addition/mtz/")
        add("addition/transform_config.xml")
        add("addition/transform_config2.xml")
    }

    fun matchesAnyPrefix(path: String, prefixes: List<String>): Boolean {
        return prefixes.any { prefix ->
            if (prefix.endsWith('/')) path.startsWith(prefix) else path == prefix
        }
    }

    fun encodeUrlPath(path: String): String {
        return path.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
    }
}

/**
 * GitHub 端点与镜像解析器：
 * - 严格保证 GitHub Token 只发送至官方 api.github.com / raw.githubusercontent.com，绝不泄露给第三方镜像
 * - 兼容代理前缀形态与 jsDelivr `@commit/path` 引用形态
 */
class GitHubEndpointResolver(
    private val config: BuildConfigState,
    private val repoOwner: String = GitHubIconRepository.DEFAULT_OWNER,
    private val repoName: String = GitHubIconRepository.DEFAULT_REPO,
) {
    private val defaultApiBase = "https://api.github.com/repos/$repoOwner/$repoName"
    private val defaultRawBase = "https://raw.githubusercontent.com/$repoOwner/$repoName"
    private val defaultSiteBase = "https://github.com/$repoOwner/$repoName"

    val apiBase: String
        get() = when (config.mirrorPreset) {
            MirrorPreset.CUSTOM -> normalizePrefix(config.apiMirrorPrefix)?.let { prefix ->
                if (prefix.contains("/repos/")) prefix else "$prefix/$defaultApiBase"
            } ?: defaultApiBase
            else -> config.mirrorPreset.apiBase ?: defaultApiBase
        }

    val rawBase: String
        get() = when (config.mirrorPreset) {
            MirrorPreset.CUSTOM -> normalizePrefix(config.rawMirrorPrefix, keepTrailingAt = true)?.let { prefix ->
                if (prefix.endsWith("@") || prefix.contains(repoName)) prefix else "$prefix/$defaultRawBase"
            } ?: defaultRawBase
            else -> config.mirrorPreset.rawBase ?: defaultRawBase
        }

    val siteBase: String
        get() = config.mirrorPreset.siteBase ?: defaultSiteBase

    fun apiUrl(subPath: String): String = "$apiBase/${subPath.trimStart('/')}"

    fun atomFeedUrl(branch: String): String = "$siteBase/commits/$branch.atom"

    fun rawFileUrl(commitSha: String, repoPath: String): String {
        val encoded = RepositoryPathRules.encodeUrlPath(repoPath)
        val base = rawBase
        return if (base.endsWith("@")) {
            "$base$commitSha/$encoded"
        } else {
            "${base.trimEnd('/')}/$commitSha/$encoded"
        }
    }

    fun authTokenForUrl(url: String): String? {
        val clean = config.githubToken.trim()
        if (clean.isEmpty()) return null
        val isOfficial = url.startsWith("https://api.github.com/") ||
            url.startsWith("https://raw.githubusercontent.com/")
        return if (isOfficial) clean else null
    }

    private fun normalizePrefix(raw: String, keepTrailingAt: Boolean = false): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val normalized = if (keepTrailingAt && trimmed.endsWith("@")) trimmed else trimmed.trimEnd('/')
        return normalized.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }
}

/**
 * 无服务端单机 GitHub 增量同步仓库（修复上游目录映射、跨主题缓存误删、镜像令牌泄露与日志 404 问题）
 */
class GitHubIconRepository(
    private val cacheRootDir: File,
    private val repoOwner: String = DEFAULT_OWNER,
    private val repoName: String = DEFAULT_REPO,
    private val branch: String = DEFAULT_BRANCH,
) {
    companion object {
        const val DEFAULT_OWNER = "pzcn"
        const val DEFAULT_REPO = "Perfect-Icons-Completion-Project"
        const val DEFAULT_BRANCH = "main"
        private const val MAX_RETRY_PER_FILE = 3

        private const val BACKPORT_DYN_SYNC_KEY = "_backport_hyper_dyn_"

        private val KNOWN_DYNAMIC_APP_LABELS = mapOf(
            "com.android.calendar" to "系统日历 (com.android.calendar)",
            "com.xiaomi.calendar" to "小米日历 (com.xiaomi.calendar)",
            "com.android.deskclock" to "时钟 (com.android.deskclock)",
            "com.miui.weather2" to "天气 (com.miui.weather2)",
            "com.miui.player" to "小米音乐 (com.miui.player)",
            "com.android.settings" to "系统设置 · 经典退出动画 (com.android.settings)",
            "com.android.camera" to "相机 · 经典退出动画 (com.android.camera)",
            "com.miui.gallery" to "小米相册 · 经典退出动画 (com.miui.gallery)",
            "com.android.fileexplorer" to "文件管理 · 经典退出动画 (com.android.fileexplorer)",
            "com.mi.android.globalFileexplorer" to "国际版文件管理 (com.mi.android.globalFileexplorer)",
            "com.miui.securitycenter" to "手机管家 · 经典退出动画 (com.miui.securitycenter)",
            "com.miui.notes" to "笔记 · 经典退出动画 (com.miui.notes)",
            "com.android.browser" to "浏览器 · 经典退出动画 (com.android.browser)",
            "com.mi.globalbrowser" to "国际版浏览器 (com.mi.globalbrowser)",
            "com.android.mms" to "短信 · 经典退出动画 (com.android.mms)",
            "com.android.soundrecorder" to "录音机 · 经典退出动画 (com.android.soundrecorder)",
            "com.android.contacts.activities.TwelveKeyDialer" to "电话拨号 · 经典退出动画 (TwelveKeyDialer)",
            "com.miui.compass" to "指南针 (com.miui.compass)",
            "com.miui.calculator" to "计算器 (com.miui.calculator)",
            "com.android.thememanager" to "主题壁纸 (com.android.thememanager)",
            "com.tencent.mm" to "微信 (com.tencent.mm)",
            "com.tencent.mobileqq" to "QQ (com.tencent.mobileqq)",
            "com.tencent.minihd.qq" to "QQ HD (com.tencent.minihd.qq)",
            "com.netease.cloudmusic" to "网易云音乐 (com.netease.cloudmusic)",
            "com.tencent.qqmusic" to "QQ音乐 (com.tencent.qqmusic)",
            "com.apple.android.music" to "Apple Music (com.apple.android.music)",
            "com.hihonor.cloudmusic" to "荣耀音乐 (com.hihonor.cloudmusic)",
            "com.autonavi.minimap" to "高德地图 (com.autonavi.minimap)",
            "com.baidu.BaiduMap" to "百度地图 (com.baidu.BaiduMap)",
            "org.telegram.messenger" to "Telegram (org.telegram.messenger)",
            "org.telegram.messenger.web" to "Telegram Web版 (org.telegram.messenger.web)",
            "com.android.vending.AssetBrowserActivity" to "Google Play 商店",
        )
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun cacheFilesDir(): File = File(cacheRootDir, "repo_files").apply { mkdirs() }

    /**
     * 检查最新 commit：
     * - 未配置 Token 时优先走零配额 Atom Feed，失败再回退 Commits API；配置 Token 时走带 ETag 的 Commits API
     * - 若本地已缓存同一 commit 但切换了尚未同步过的新主题目录，也会返回目标 commit 触发按需补下
     */
    suspend fun fetchLatestCommit(
        config: BuildConfigState,
        currentIndex: LocalCacheIndex,
    ): Triple<String, String, String>? = withContext(Dispatchers.IO) {
        val resolver = GitHubEndpointResolver(config, repoOwner, repoName)
        val requiredThemeKey = config.stylePreset.repoThemeId ?: "_pure_"
        val backportSatisfied = !config.restoreClassicSystemDynamicIcons ||
            BACKPORT_DYN_SYNC_KEY in currentIndex.syncedThemes
        val themeAlreadySynced = requiredThemeKey in currentIndex.syncedThemes && backportSatisfied

        if (config.githubToken.isBlank()) {
            val atomEntries = runCatching { fetchAtomEntries(resolver) }.getOrNull()
            val head = atomEntries?.firstOrNull()
            if (head != null && head.shaShort.length >= 40) {
                if (head.shaShort == currentIndex.commitSha && themeAlreadySynced && hasRequiredLocalFiles(config)) {
                    return@withContext null
                }
                return@withContext Triple(head.shaShort, head.date, currentIndex.etag)
            }
        }

        val url = resolver.apiUrl("commits/$branch")
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HyperOS4-Perfect-Icons/4.1")
        resolver.authTokenForUrl(url)?.let { token ->
            builder.header("Authorization", "Bearer $token")
        }
        if (currentIndex.etag.isNotBlank() && themeAlreadySynced && hasRequiredLocalFiles(config)) {
            builder.header("If-None-Match", currentIndex.etag)
        }

        client.newCall(builder.build()).execute().use { response ->
            when (response.code) {
                304 -> null
                403, 429 -> throw RateLimitException("GitHub API 达到访问速率限制 (HTTP ${response.code})")
                in 200..299 -> {
                    val body = response.body?.string().orEmpty()
                    val parsed = json.decodeFromString<GitHubCommitResponse>(body)
                    val newEtag = response.header("ETag").orEmpty()
                    if (parsed.sha == currentIndex.commitSha && themeAlreadySynced && hasRequiredLocalFiles(config)) {
                        null
                    } else {
                        Triple(parsed.sha, parsed.commit.committer.date, newEtag)
                    }
                }
                else -> throw IOException("检查更新失败: HTTP ${response.code}")
            }
        }
    }

    private fun hasRequiredLocalFiles(config: BuildConfigState): Boolean {
        val root = cacheFilesDir()
        if (!File(root, "icons").isDirectory) return false
        if (!File(root, "addition/mtz/description.xml").isFile) return false
        if (!File(root, "addition/transform_config2.xml").isFile) return false
        val themeId = config.stylePreset.repoThemeId
        if (!themeId.isNullOrBlank() && !File(root, "themes/$themeId").isDirectory) return false
        if (config.restoreClassicSystemDynamicIcons && !File(root, "themes/Hyper/layer_animating_icons").isDirectory) {
            return false
        }
        return true
    }

    suspend fun computeSyncPlan(
        config: BuildConfigState,
        currentIndex: LocalCacheIndex,
        targetCommitSha: String,
        targetCommitDate: String,
        newEtag: String,
    ): SyncDiffPlan = withContext(Dispatchers.IO) {
        val resolver = GitHubEndpointResolver(config, repoOwner, repoName)
        val treeUrl = resolver.apiUrl("git/trees/$targetCommitSha?recursive=1")
        val builder = Request.Builder()
            .url(treeUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HyperOS4-Perfect-Icons/4.1")
        resolver.authTokenForUrl(treeUrl)?.let { token ->
            builder.header("Authorization", "Bearer $token")
        }

        val treeResp = client.newCall(builder.build()).execute().use { response ->
            when (response.code) {
                403, 429 -> throw RateLimitException("GitHub Trees API 限流 (HTTP ${response.code})")
                in 200..299 -> {
                    val body = response.body?.string().orEmpty()
                    json.decodeFromString<GitHubTreeResponse>(body)
                }
                else -> throw IOException("拉取文件树失败: HTTP ${response.code}")
            }
        }

        if (treeResp.truncated) {
            throw IOException("GitHub 返回的文件树被截断 (truncated=true)，为保证缓存完整性已中止清理")
        }

        val activePrefixes = RepositoryPathRules.requiredPrefixes(
            repoThemeId = config.stylePreset.repoThemeId,
            restoreClassicSystemDynamicIcons = config.restoreClassicSystemDynamicIcons,
        )
        val relevantBlobs = treeResp.tree.filter { entry ->
            entry.type == "blob" &&
                RepositoryPathRules.isValidRepoPath(entry.path) &&
                RepositoryPathRules.matchesAnyPrefix(entry.path, activePrefixes)
        }

        val activeRemoteMap = relevantBlobs.associate { it.path to it.sha }
        val filesRoot = cacheFilesDir()

        val toDownload = relevantBlobs.filter { entry ->
            val cachedSha = currentIndex.files[entry.path]
            val localFile = File(filesRoot, entry.path)
            cachedSha != entry.sha || !GitBlobVerifier.verify(localFile, entry.sha, entry.size)
        }

        // 仅清理当前同步前缀范围内被远端删除的文件，保留用户已缓存的其他 themes/<other>/ 目录免重复下载
        val toDelete = currentIndex.files.keys.filter { cachedPath ->
            RepositoryPathRules.matchesAnyPrefix(cachedPath, activePrefixes) && cachedPath !in activeRemoteMap
        }

        val preservedOtherThemes = currentIndex.files.filterKeys { cachedPath ->
            !RepositoryPathRules.matchesAnyPrefix(cachedPath, activePrefixes) && File(filesRoot, cachedPath).isFile
        }
        val mergedEntries = preservedOtherThemes + activeRemoteMap

        // 统计已适配第三方应用包数量（icons/<pkg>/...）
        val adaptedPackages = treeResp.tree.asSequence()
            .filter { it.type == "blob" && it.path.startsWith("icons/") }
            .mapNotNull { it.path.removePrefix("icons/").substringBefore('/', "").takeIf(String::isNotEmpty) }
            .toSet()

        // 统计可用动态图标包名列表
        val dynamicPkgs = relevantBlobs.asSequence()
            .mapNotNull { entry ->
                val p = entry.path
                when {
                    p.startsWith("themes/common/layer_animating_icons/") ->
                        p.removePrefix("themes/common/layer_animating_icons/").substringBefore('/', "")
                    p.contains("/layer_animating_icons/") ->
                        p.substringAfter("/layer_animating_icons/").substringBefore('/', "")
                    else -> ""
                }.takeIf { it.isNotEmpty() && !it.endsWith(".gitkeep") }
            }
            .distinct()
            .sorted()
            .toList()

        SyncDiffPlan(
            targetCommitSha = targetCommitSha,
            targetCommitDate = targetCommitDate,
            etag = newEtag,
            activePrefixes = activePrefixes,
            toDownload = toDownload,
            toDelete = toDelete,
            mergedEntries = mergedEntries,
            adaptedIconCount = adaptedPackages.size,
            dynamicPackages = dynamicPkgs,
        )
    }

    suspend fun executeSyncPlan(
        plan: SyncDiffPlan,
        config: BuildConfigState,
        previousIndex: LocalCacheIndex,
        onProgress: (downloadedBytes: Long, totalBytes: Long, doneFiles: Int, totalFiles: Int) -> Unit,
    ): LocalCacheIndex = coroutineScope {
        val resolver = GitHubEndpointResolver(config, repoOwner, repoName)
        val filesRoot = cacheFilesDir()
        plan.toDelete.forEach { rel ->
            if (RepositoryPathRules.isValidRepoPath(rel)) {
                File(filesRoot, rel).delete()
            }
        }

        val totalBytes = plan.toDownload.sumOf { it.size.coerceAtLeast(1L) }
        val totalFiles = plan.toDownload.size
        val downloadedBytes = AtomicLong(0L)
        val doneFiles = AtomicInteger(0)
        val semaphore = Semaphore(config.downloadConcurrency.coerceIn(2, 8))

        suspend fun runBatch(items: List<GitHubTreeEntry>): List<GitHubTreeEntry> {
            val jobs = items.map { entry ->
                async(Dispatchers.IO) {
                    ensureActive()
                    semaphore.withPermit {
                        ensureActive()
                        val ok = downloadWithRetry(
                            resolver = resolver,
                            commitSha = plan.targetCommitSha,
                            entry = entry,
                            targetFile = File(filesRoot, entry.path),
                        )
                        if (ok) {
                            val bytesNow = downloadedBytes.addAndGet(entry.size.coerceAtLeast(1L))
                            val countNow = doneFiles.incrementAndGet()
                            onProgress(bytesNow, totalBytes, countNow, totalFiles)
                            null
                        } else {
                            entry
                        }
                    }
                }
            }
            return jobs.awaitAll().filterNotNull()
        }

        if (plan.toDownload.isNotEmpty()) {
            val firstRoundFailed = runBatch(plan.toDownload)
            if (firstRoundFailed.isNotEmpty()) {
                val finalFailed = runBatch(firstRoundFailed)
                if (finalFailed.isNotEmpty()) {
                    throw IOException("仍有 ${finalFailed.size} 个图标文件下载或 SHA-1 校验失败（示例：${finalFailed.first().path}），请切换镜像或重试")
                }
            }
        }

        val themeKey = config.stylePreset.repoThemeId ?: "_pure_"
        val addedKeys = buildSet {
            add(themeKey)
            if (config.restoreClassicSystemDynamicIcons) add(BACKPORT_DYN_SYNC_KEY)
        }
        val syncedThemes = if (previousIndex.commitSha == plan.targetCommitSha) {
            previousIndex.syncedThemes + addedKeys
        } else {
            addedKeys
        }

        LocalCacheIndex(
            commitSha = plan.targetCommitSha,
            commitDateIso = plan.targetCommitDate,
            etag = plan.etag,
            adaptedIconCount = plan.adaptedIconCount,
            syncedThemes = syncedThemes,
            dynamicPackages = plan.dynamicPackages,
            files = plan.mergedEntries,
        )
    }

    private suspend fun downloadWithRetry(
        resolver: GitHubEndpointResolver,
        commitSha: String,
        entry: GitHubTreeEntry,
        targetFile: File,
    ): Boolean {
        val rawUrl = resolver.rawFileUrl(commitSha, entry.path)
        var backoffMs = 400L

        repeat(MAX_RETRY_PER_FILE) { attempt ->
            try {
                val reqBuilder = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", "HyperOS4-Perfect-Icons/4.1")
                resolver.authTokenForUrl(rawUrl)?.let { token ->
                    reqBuilder.header("Authorization", "Bearer $token")
                }
                client.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val bytes = response.body?.bytes() ?: return@use
                        if (GitBlobVerifier.verify(bytes, entry.sha, entry.size)) {
                            targetFile.parentFile?.mkdirs()
                            val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
                            tempFile.writeBytes(bytes)
                            if (!tempFile.renameTo(targetFile)) {
                                tempFile.copyTo(targetFile, overwrite = true)
                                tempFile.delete()
                            }
                            return true
                        }
                    }
                }
            } catch (_: IOException) {
                // 指数退避重试
            }
            if (attempt < MAX_RETRY_PER_FILE - 1) {
                delay(backoffMs)
                backoffMs *= 2
            }
        }
        return false
    }

    /**
     * 扫描本地缓存中当前主题可用的全部动态图标应用
     */
    fun listCachedDynamicApps(config: BuildConfigState, index: LocalCacheIndex): List<DynamicAppItem> {
        val root = cacheFilesDir()
        val pkgs = linkedSetOf<String>()
        pkgs.addAll(index.dynamicPackages)

        val commonDir = File(root, "themes/common/layer_animating_icons")
        commonDir.listFiles()?.filter { it.isDirectory }?.forEach { pkgs.add(it.name) }

        config.stylePreset.repoThemeId?.let { themeId ->
            val themeDyn = File(root, "themes/$themeId/layer_animating_icons")
            themeDyn.listFiles()?.filter { it.isDirectory }?.forEach { pkgs.add(it.name) }
        }

        if (config.restoreClassicSystemDynamicIcons) {
            val backportDyn = File(root, "themes/Hyper/layer_animating_icons")
            backportDyn.listFiles()?.filter { it.isDirectory }?.forEach { pkgs.add(it.name) }
        }

        if (pkgs.isEmpty()) {
            pkgs.addAll(KNOWN_DYNAMIC_APP_LABELS.keys)
        }

        return pkgs.sorted().map { pkg ->
            DynamicAppItem(
                packageName = pkg,
                label = KNOWN_DYNAMIC_APP_LABELS[pkg] ?: pkg,
            )
        }
    }

    /**
     * 获取仓库真实提交更新日志（优先零限额 Atom Feed，回退 Commits API，修复上游 Coding 停服与 CHANGELOG.md 404 问题）
     */
    suspend fun fetchChangelogEntries(config: BuildConfigState): List<ChangelogEntry> = withContext(Dispatchers.IO) {
        val resolver = GitHubEndpointResolver(config, repoOwner, repoName)
        runCatching { fetchAtomEntries(resolver) }
            .recoverCatching { fetchCommitsApiChangelog(resolver) }
            .getOrElse { emptyList() }
    }

    private fun fetchAtomEntries(resolver: GitHubEndpointResolver): List<ChangelogEntry> {
        val req = Request.Builder()
            .url(resolver.atomFeedUrl(branch))
            .header("User-Agent", "HyperOS4-Perfect-Icons/4.1")
            .build()
        val xml = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Atom feed HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        return parseAtomFeed(xml)
    }

    private fun fetchCommitsApiChangelog(resolver: GitHubEndpointResolver): List<ChangelogEntry> {
        val url = resolver.apiUrl("commits?sha=$branch&per_page=25")
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HyperOS4-Perfect-Icons/4.1")
        resolver.authTokenForUrl(url)?.let { builder.header("Authorization", "Bearer $it") }
        val body = client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Commits API HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val list = json.decodeFromString<List<GitHubCommitResponse>>(body)
        return list.map { c ->
            ChangelogEntry(
                date = c.commit.committer.date.ifBlank { c.commit.author.date }.take(16).replace('T', ' '),
                shaShort = c.sha,
                title = c.commit.message.lineSequence().firstOrNull()?.trim().orEmpty().ifBlank { "图标资源更新" },
                author = c.commit.author.name.ifBlank { c.commit.committer.name },
            )
        }
    }

    internal fun parseAtomFeed(xml: String): List<ChangelogEntry> {
        if (Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE).containsMatchIn(xml)) {
            throw IOException("Atom XML 含非法实体声明")
        }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val nodes = doc.documentElement.getElementsByTagName("entry")
        val list = ArrayList<ChangelogEntry>(nodes.length)
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val idText = el.getElementsByTagName("id").item(0)?.textContent?.trim().orEmpty()
            val linkHref = (el.getElementsByTagName("link").item(0) as? Element)?.getAttribute("href").orEmpty()
            val fullSha = Regex("([0-9a-f]{40})", RegexOption.IGNORE_CASE)
                .find("$idText $linkHref")?.groupValues?.getOrNull(1).orEmpty()
            val title = el.getElementsByTagName("title").item(0)?.textContent?.trim().orEmpty()
            val updated = el.getElementsByTagName("updated").item(0)?.textContent?.trim().orEmpty()
            val authorEl = el.getElementsByTagName("author").item(0) as? Element
            val author = authorEl?.getElementsByTagName("name")?.item(0)?.textContent?.trim().orEmpty()
            if (fullSha.isNotEmpty() || title.isNotEmpty()) {
                list.add(
                    ChangelogEntry(
                        date = updated.take(16).replace('T', ' '),
                        shaShort = fullSha.ifBlank { "unknown" },
                        title = title.ifBlank { "图标库同步提交" },
                        author = author.ifBlank { "Perfect Icons Team" },
                    )
                )
            }
        }
        return list
    }
}
