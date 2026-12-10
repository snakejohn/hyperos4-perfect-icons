package com.hyperos4.perfecticons.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import com.hyperos4.perfecticons.MainActivity
import com.hyperos4.perfecticons.R
import com.hyperos4.perfecticons.data.model.BuildPhase
import com.hyperos4.perfecticons.data.model.BuildProgress
import com.hyperos4.perfecticons.data.model.OutputFormat
import com.hyperos4.perfecticons.data.network.GitHubIconRepository
import com.hyperos4.perfecticons.data.network.RateLimitException
import com.hyperos4.perfecticons.data.prefs.AppPreferences
import com.hyperos4.perfecticons.domain.assembler.IconAssembler
import com.hyperos4.perfecticons.domain.assembler.ModuleZipPackager
import com.hyperos4.perfecticons.domain.assembler.MtzPackager
import com.hyperos4.perfecticons.domain.assembler.SafExporter
import com.hyperos4.perfecticons.domain.graphics.HyperOs4HighlightEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BuildProgressBus {
    private val _progress = MutableStateFlow(BuildProgress())
    val progress: StateFlow<BuildProgress> = _progress.asStateFlow()

    fun update(value: BuildProgress) {
        _progress.value = value
    }

    fun reset() {
        _progress.value = BuildProgress()
    }
}

class BuildForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "hyperos4_build_channel"
        private const val NOTIFICATION_ID = 4001
        private const val EXTRA_FORMAT = "extra_format"
        private const val EXTRA_USE_CACHE_ONLY = "extra_use_cache_only"
        private const val ACTION_START = "com.hyperos4.perfecticons.action.START"
        private const val ACTION_CANCEL = "com.hyperos4.perfecticons.action.CANCEL"

        fun startBuild(context: Context, format: OutputFormat, useCacheOnly: Boolean = false) {
            val intent = Intent(context, BuildForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_FORMAT, format.name)
                putExtra(EXTRA_USE_CACHE_ONLY, useCacheOnly)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelBuild(context: Context) {
            val intent = Intent(context, BuildForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                currentJob?.cancel()
                val oldLogs = BuildProgressBus.progress.value.logs
                BuildProgressBus.update(
                    BuildProgress(
                        phase = BuildPhase.CANCELLED,
                        detail = "任务已取消",
                        logs = oldLogs + timestampLog("用户取消了当前构建任务"),
                    )
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_START -> {
                val formatName = intent.getStringExtra(EXTRA_FORMAT) ?: OutputFormat.MTZ.name
                val format = runCatching { OutputFormat.valueOf(formatName) }.getOrDefault(OutputFormat.MTZ)
                val useCacheOnly = intent.getBooleanExtra(EXTRA_USE_CACHE_ONLY, false)

                val notification = buildNotification("准备启动澎湃OS 4 图标装配…", 0, 100, true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                currentJob?.cancel()
                currentJob = serviceScope.launch {
                    runPipeline(format, useCacheOnly)
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runPipeline(format: OutputFormat, useCacheOnly: Boolean) {
        val prefs = AppPreferences(applicationContext)
        val repo = GitHubIconRepository(cacheRootDir = cacheDir)
        val exporter = SafExporter(applicationContext)
        val workRoot = File(cacheDir, "build_work").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val logs = mutableListOf<String>()

        fun appendLog(msg: String): List<String> {
            logs.add(timestampLog(msg))
            if (logs.size > 60) logs.removeAt(0)
            return logs.toList()
        }

        try {
            val config = prefs.getConfig()
            var index = prefs.loadCacheIndex()
            appendLog("启动任务：${format.displayName}（风格：${config.stylePreset.displayName}）")

            if (!useCacheOnly) {
                publish(
                    BuildProgress(
                        phase = BuildPhase.CHECKING_UPDATE,
                        detail = "检查图标库更新（${config.mirrorPreset.displayName}）…",
                        logs = appendLog("检查上游仓库最新提交…"),
                    )
                )
                val latest = repo.fetchLatestCommit(config, index)
                if (latest != null) {
                    val (commitSha, commitDate, etag) = latest
                    publish(
                        BuildProgress(
                            phase = BuildPhase.CHECKING_UPDATE,
                            detail = "拉取 Git Trees 清单并比对 blob SHA…",
                            logs = appendLog("发现目标版本 ${commitSha.take(10)}，正在计算增量差异…"),
                        )
                    )
                    val plan = repo.computeSyncPlan(config, index, commitSha, commitDate, etag)
                    appendLog("需下载 ${plan.toDownload.size} 个文件，清理 ${plan.toDelete.size} 个过期文件")
                    index = repo.executeSyncPlan(plan, config, index) { doneBytes, totalBytes, doneFiles, totalFiles ->
                        publish(
                            BuildProgress(
                                phase = BuildPhase.DOWNLOADING,
                                detail = "已下载 $doneFiles / $totalFiles 个文件",
                                completedBytes = doneBytes,
                                totalBytes = totalBytes,
                                completedItems = doneFiles,
                                totalItems = totalFiles,
                                logs = logs.toList(),
                            )
                        )
                    }
                    prefs.saveCacheIndex(index)
                } else {
                    appendLog("本地缓存已是最新 (${index.commitSha.take(10)})，跳过网络下载")
                }
            } else {
                if (index.files.isEmpty()) {
                    throw IllegalStateException("本地尚无已校验的图标缓存，请先联网同步一次")
                }
                appendLog("使用离线缓存模式构建 (${index.commitSha.take(10)})")
            }

            // 镜像用户 SAF 自定义目录
            val customStaging = config.customIconsTreeUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
                appendLog("读取 SAF 自定义图标目录…")
                val staging = File(workRoot, "custom_icons").apply { mkdirs() }
                copySafTreeToLocal(Uri.parse(uriStr), staging)
                staging
            }

            // 执行澎湃OS 4 本地装配与高光边框/柔光玻璃引擎
            val assembleWorkDir = File(workRoot, "assemble_stage")
            val assembler = IconAssembler(highlightEngine = HyperOs4HighlightEngine())
            val assembled = assembler.assemble(
                repoCacheDir = repo.cacheFilesDir(),
                workRootDir = assembleWorkDir,
                config = config,
                customIconsStagingDir = customStaging,
                onStageMessage = { msg ->
                    publish(
                        BuildProgress(
                            phase = BuildPhase.ASSEMBLING,
                            detail = msg,
                            logs = appendLog(msg),
                        )
                    )
                },
                onHighlightProgress = { done, total ->
                    publish(
                        BuildProgress(
                            phase = BuildPhase.PROCESSING_HIGHLIGHT,
                            detail = "柔光玻璃与高光处理：$done / $total",
                            completedItems = done,
                            totalItems = total,
                            logs = logs.toList(),
                        )
                    )
                },
            )

            // 打包产物
            publish(
                BuildProgress(
                    phase = BuildPhase.PACKAGING,
                    detail = "正在打包 ${format.displayName}…",
                    logs = appendLog("正在打包 ${format.displayName}…"),
                )
            )
            val now = Date()
            val versionTag = SimpleDateFormat("yyyyMMddHHmm", Locale.US).format(now)
            val versionCode = SimpleDateFormat("yyyyMMdd", Locale.US).format(now).toInt()
            val fileName = exporter.buildArtifactFileName(config, format)
            val stagedArtifact = File(workRoot, fileName)

            when (format) {
                OutputFormat.MTZ -> MtzPackager().packageMtz(
                    workspace = assembled,
                    repoCacheDir = repo.cacheFilesDir(),
                    stagingDir = File(workRoot, "mtz_stage"),
                    outputMtzFile = stagedArtifact,
                    config = config,
                    versionTag = versionTag,
                )
                OutputFormat.ROOT_MODULE -> ModuleZipPackager().packageModuleZip(
                    workspace = assembled,
                    stagingDir = File(workRoot, "module_stage"),
                    outputZipFile = stagedArtifact,
                    config = config,
                    versionTag = versionTag,
                    versionCode = versionCode,
                )
            }

            // SAF 导出
            publish(
                BuildProgress(
                    phase = BuildPhase.EXPORTING,
                    detail = "正在写入输出目录：$fileName",
                    logs = appendLog("导出产物：$fileName"),
                )
            )
            val exportedUri = exporter.exportFile(
                sourceFile = stagedArtifact,
                fileName = fileName,
                treeUriString = config.outputDirTreeUri,
            )

            publish(
                BuildProgress(
                    phase = BuildPhase.COMPLETED,
                    detail = "已生成：$fileName",
                    logs = appendLog("构建成功：$fileName"),
                    outputFileName = fileName,
                    outputUriString = exportedUri.toString(),
                )
            )
        } catch (_: CancellationException) {
            publish(
                BuildProgress(
                    phase = BuildPhase.CANCELLED,
                    detail = "已取消装配",
                    logs = appendLog("任务已取消"),
                )
            )
        } catch (rate: RateLimitException) {
            val hasCache = prefs.loadCacheIndex().files.isNotEmpty()
            publish(
                BuildProgress(
                    phase = BuildPhase.RATE_LIMITED,
                    detail = rate.message ?: "GitHub API 限流",
                    logs = appendLog("触发限流：${rate.message}"),
                    errorMessage = rate.message,
                    canFallbackToCache = hasCache,
                )
            )
        } catch (t: Throwable) {
            publish(
                BuildProgress(
                    phase = BuildPhase.FAILED,
                    detail = t.message ?: "未知错误",
                    logs = appendLog("执行失败：${t.message ?: t.javaClass.simpleName}"),
                    errorMessage = t.message,
                )
            )
        } finally {
            workRoot.deleteRecursively()
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private fun copySafTreeToLocal(treeUri: Uri, targetDir: File) {
        val rootDoc = DocumentFile.fromTreeUri(applicationContext, treeUri) ?: return
        fun copyRecursive(doc: DocumentFile, destDir: File) {
            doc.listFiles().forEach { child ->
                val name = child.name ?: return@forEach
                if (name == "." || name == ".." || name.contains('/') || name.contains('\\')) return@forEach
                if (child.isDirectory) {
                    val sub = File(destDir, name).apply { mkdirs() }
                    copyRecursive(child, sub)
                } else if (child.isFile) {
                    val destFile = File(destDir, name)
                    contentResolver.openInputStream(child.uri)?.use { input ->
                        destFile.outputStream().buffered().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
        copyRecursive(rootDoc, targetDir)
    }

    private fun timestampLog(msg: String): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        return "[$time] $msg"
    }

    private fun publish(progress: BuildProgress) {
        BuildProgressBus.update(progress)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pct = (progress.fraction * 100).toInt()
        val indeterminate = progress.phase in setOf(
            BuildPhase.CHECKING_UPDATE,
            BuildPhase.ASSEMBLING,
            BuildPhase.PACKAGING,
            BuildPhase.EXPORTING,
        )
        nm.notify(
            NOTIFICATION_ID,
            buildNotification("${progress.phase.label} ${progress.detail}", pct, 100, indeterminate),
        )
    }

    private fun buildNotification(text: String, progress: Int, max: Int, indeterminate: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pendingOpen)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, indeterminate)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_build),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_build_desc)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
