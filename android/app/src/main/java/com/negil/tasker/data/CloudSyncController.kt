package com.negil.tasker.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.negil.tasker.sync.CloudSyncService

enum class CloudSyncAction { SEND, RECEIVE }

data class CloudSyncState(
    val running: Boolean = false,
    val action: CloudSyncAction? = null,
    val provider: String? = null,
    val stage: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val message: String? = null,
    val error: Boolean = false,
    val startedAt: Long = 0L,
    val completedAt: Long = 0L,
    val dataChangedAt: Long = 0L,
    val manifest: CloudManifest? = null,
    val localVersion: Int = -1,
    val pendingWarning: String? = null,
) {
    val progress: Float
        get() = when {
            bytesTotal > 0L -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            total > 0 -> (done.toFloat() / total).coerceIn(0f, 1f)
            else -> 0f
        }
}

object CloudSyncController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CloudSyncState())
    val state: StateFlow<CloudSyncState> = _state

    @Synchronized
    fun start(
        context: Context,
        provider: String,
        action: CloudSyncAction,
        lazyAttachments: Boolean,
    ): Boolean {
        if (_state.value.running) return false
        val appContext = context.applicationContext
        _state.value = CloudSyncState(
            running = true,
            action = action,
            provider = "sftp",
            stage = "Подготовка",
            startedAt = System.currentTimeMillis(),
        )
        runCatching { CloudSyncService.start(appContext) }
            .onFailure { Log.w("TaskerSync", "Не удалось запустить foreground service", it) }
        scope.launch {
            var repository: TaskerRepository? = null
            try {
                repository = TaskerRepository(appContext)
                val repo = repository
                val sftp = SftpSync(
                    appContext,
                    repo,
                    appContext.getSharedPreferences("tasker_cloud", Context.MODE_PRIVATE),
                )
                val startFingerprint = repo.localDataFingerprint()
                val report: (SyncProgressInfo) -> Unit = { info ->
                    _state.update {
                        it.copy(
                            stage = info.stage,
                            done = info.done,
                            total = info.total,
                            bytesDone = info.bytesDone,
                            bytesTotal = info.bytesTotal,
                        )
                    }
                }
                when (action) {
                    CloudSyncAction.SEND -> {
                        val manifest = sftp.send(report)
                        val endFingerprint = repo.localDataFingerprint()
                        sftp.recordSync(
                            manifest.version,
                            if (endFingerprint == startFingerprint) endFingerprint else startFingerprint,
                        )
                        _state.value = CloudSyncState(
                            running = false,
                            action = action,
                            provider = "sftp",
                            done = 1,
                            total = 1,
                            message = "Отправлено · версия ${manifest.version}",
                            completedAt = System.currentTimeMillis(),
                            manifest = manifest,
                            localVersion = manifest.version,
                        )
                    }

                    CloudSyncAction.RECEIVE -> {
                        val result = sftp.receive(lazyAttachments, report)
                        val manifest = sftp.lastManifest
                        manifest?.let {
                            sftp.recordSync(it.version, repo.localDataFingerprint())
                        }
                        val suffix = if (result.lazy) {
                            "вложения по запросу: ${result.total}"
                        } else {
                            "файлов: ${result.downloaded}"
                        }
                        _state.value = CloudSyncState(
                            running = false,
                            action = action,
                            provider = "sftp",
                            done = 1,
                            total = 1,
                            message = "Скачано · $suffix",
                            completedAt = System.currentTimeMillis(),
                            dataChangedAt = System.currentTimeMillis(),
                            manifest = manifest,
                            localVersion = manifest?.version ?: -1,
                        )
                    }
                }
            } catch (error: Exception) {
                _state.value = _state.value.copy(
                    running = false,
                    stage = "",
                    error = true,
                    message = error.message ?: error.javaClass.simpleName,
                    completedAt = System.currentTimeMillis(),
                )
            } finally {
                repository?.close()
            }
        }
        return true
    }
}
