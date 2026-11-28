package com.negil.tasker.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.negil.tasker.data.CloudManifest
import com.negil.tasker.data.CloudReceiveResult
import com.negil.tasker.data.CloudSyncManager
import com.negil.tasker.data.GoogleCloud
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.data.YandexInfo
import com.negil.tasker.ui.model.AttachmentStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CloudKind(val label: String) {
    YANDEX("Яндекс Диск"),
    GOOGLE("Google Диск"),
}

private enum class CloudAction {
    SEND, RECEIVE,
}

@Composable
fun CloudSyncSection(
    repository: TaskerRepository,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val cloud = remember(context, repository) { CloudSyncManager(context, repository) }
    val google = remember(context, repository) {
        GoogleCloud(
            context,
            repository,
            context.getSharedPreferences("tasker_cloud", Context.MODE_PRIVATE),
        )
    }
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(CloudKind.YANDEX) }
    var yandexToken by remember { mutableStateOf(cloud.yandexToken()) }
    var googleId by remember { mutableStateOf(google.clientId) }
    var googleSecret by remember { mutableStateOf(google.clientSecret) }
    var yandexEditing by remember { mutableStateOf(cloud.yandexToken().isBlank()) }
    var googleEditing by remember { mutableStateOf(!google.connected) }
    var lazyAttachments by remember { mutableStateOf(cloud.lazyAttachments()) }
    var localStats by remember { mutableStateOf(AttachmentStats(0, 0)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<YandexInfo?>(null) }
    var confirm by remember { mutableStateOf<CloudAction?>(null) }
    var lastManifest by remember { mutableStateOf<CloudManifest?>(null) }

    LaunchedEffect(repository) {
        localStats = withContext(Dispatchers.IO) { repository.attachmentStats() }
    }

    fun refreshLocalStats() {
        scope.launch {
            localStats = withContext(Dispatchers.IO) { repository.attachmentStats() }
        }
    }

    fun showResult(block: suspend () -> String) {
        if (busy) return
        scope.launch {
            busy = true
            message = null
            runCatching { block() }
                .onSuccess { message = it }
                .onFailure { message = it.message ?: it.javaClass.simpleName }
            busy = false
        }
    }

    fun send() {
        showResult {
            val manifest = if (kind == CloudKind.YANDEX) {
                cloud.setActiveProvider("yandex")
                cloud.yandexSend()
            } else {
                cloud.setActiveProvider("drive")
                google.send()
            }
            lastManifest = manifest
            "Отправлено · версия ${manifest.version}"
        }
    }

    fun receive() {
        showResult {
            val result: CloudReceiveResult = if (kind == CloudKind.YANDEX) {
                cloud.setActiveProvider("yandex")
                cloud.yandexReceive(lazyAttachments)
            } else {
                cloud.setActiveProvider("drive")
                google.receive(lazyAttachments)
            }
            onDataChanged()
            refreshLocalStats()
            var manifest = if (kind == CloudKind.YANDEX) {
                cloud.lastYandexManifest()
            } else {
                google.lastManifest
            }
            if (manifest != null && manifest.attachmentsSize == 0L) {
                val bytes = runCatching {
                    if (kind == CloudKind.YANDEX) cloud.yandexAttachmentBytes()
                    else google.attachmentBytes()
                }.getOrDefault(0)
                manifest = manifest.copy(attachmentsSize = bytes)
            }
            lastManifest = manifest
            if (result.lazy) {
                "Скачано · вложения по запросу: ${result.total}"
            } else {
                "Скачано · файлов: ${result.downloaded}"
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Icon(
                        Icons.Outlined.Cloud,
                        contentDescription = null,
                        modifier = Modifier.padding(9.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text("Синхронизация", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudKind.entries.forEach { item ->
                    FilterChip(
                        selected = kind == item,
                        onClick = {
                            kind = item
                            message = null
                            lastManifest = if (item == CloudKind.YANDEX) {
                                cloud.lastYandexManifest()
                            } else {
                                google.lastManifest
                            }
                        },
                        label = { Text(item.label) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Скачивать вложения по запросу",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Файлы появятся в заметке после нажатия, а не сразу после синхронизации.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = lazyAttachments,
                    onCheckedChange = {
                        lazyAttachments = it
                        cloud.setLazyAttachments(it)
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Вложения: ${localStats.count} · ${formatBytes(localStats.bytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            if (kind == CloudKind.YANDEX) {
                val connected = cloud.yandexToken().isNotBlank()
                if (connected && !yandexEditing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Яндекс Диск подключён",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (info != null) {
                                Text(
                                    "Занято ${formatBytes(info!!.usedSpace)} из ${formatBytes(info!!.totalSpace)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(onClick = { yandexEditing = true }) { Text("Изменить") }
                        TextButton(
                            onClick = {
                                cloud.disconnectYandex()
                                cloud.clearActiveProvider("yandex")
                                yandexToken = ""
                                yandexEditing = true
                                info = null
                                message = "Яндекс отключён"
                            },
                        ) { Text("Отключить") }
                    }
                } else {
                    OutlinedTextField(
                        value = yandexToken,
                        onValueChange = { yandexToken = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("OAuth-токен Яндекса") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                cloud.setYandexToken(yandexToken)
                                showResult {
                                    val status = cloud.yandexInfo()
                                    info = status
                                    cloud.setActiveProvider("yandex")
                                    val remote = cloud.yandexRemoteManifest()
                                    val remoteBytes = runCatching {
                                        cloud.yandexAttachmentBytes()
                                    }.getOrDefault(0)
                                    lastManifest = remote?.copy(
                                        attachmentsSize = if (remote.attachmentsSize > 0L) {
                                            remote.attachmentsSize
                                        } else {
                                            remoteBytes
                                        },
                                    )
                                    yandexEditing = false
                                    "Яндекс подключён"
                                }
                            },
                            enabled = !busy && yandexToken.isNotBlank(),
                        ) {
                            Text(if (connected) "Сохранить" else "Подключить")
                        }
                        if (connected) {
                            TextButton(
                                onClick = {
                                    yandexEditing = false
                                    yandexToken = cloud.yandexToken()
                                    message = null
                                },
                            ) { Text("Отмена") }
                        }
                    }
                    if (info != null) {
                        Text(
                            "Занято ${formatBytes(info!!.usedSpace)} из ${formatBytes(info!!.totalSpace)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            } else {
                val connected = google.connected
                if (connected && !googleEditing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Google Диск подключён",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { googleEditing = true }) { Text("Изменить") }
                        TextButton(
                            onClick = {
                                google.disconnect()
                                cloud.clearActiveProvider("drive")
                                googleEditing = true
                                message = "Google отключён"
                            },
                        ) { Text("Отключить") }
                    }
                } else {
                    OutlinedTextField(
                        value = googleId,
                        onValueChange = { googleId = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("OAuth Client ID") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = googleSecret,
                        onValueChange = { googleSecret = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("OAuth Client Secret") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                google.saveCredentials(googleId, googleSecret)
                                showResult {
                                    google.authorize()
                                    cloud.setActiveProvider("drive")
                                    googleEditing = false
                                    val remote = google.remoteManifest()
                                    val remoteBytes = runCatching {
                                        google.attachmentBytes()
                                    }.getOrDefault(0)
                                    lastManifest = remote?.copy(
                                        attachmentsSize = if (remote.attachmentsSize > 0L) {
                                            remote.attachmentsSize
                                        } else {
                                            remoteBytes
                                        },
                                    )
                                    "Google подключён"
                                }
                            },
                            enabled = !busy && googleId.isNotBlank(),
                        ) {
                            Text(if (connected) "Сохранить" else "Подключить")
                        }
                        if (connected) {
                            TextButton(
                                onClick = {
                                    googleEditing = false
                                    googleId = google.clientId
                                    googleSecret = google.clientSecret
                                    message = null
                                },
                            ) { Text("Отмена") }
                        }
                    }
                    if (connected) {
                        Text(
                            "Google подключён",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { confirm = CloudAction.SEND },
                    enabled = !busy && (if (kind == CloudKind.YANDEX) {
                        cloud.yandexToken().isNotBlank()
                    } else {
                        google.connected
                    }),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Отправить")
                }
                Button(
                    onClick = { confirm = CloudAction.RECEIVE },
                    enabled = !busy && (if (kind == CloudKind.YANDEX) {
                        cloud.yandexToken().isNotBlank()
                    } else {
                        google.connected
                    }),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Скачать")
                }
            }

            if (busy) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Обмен с Диском…", style = MaterialTheme.typography.bodySmall)
                }
            }
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.startsWith("Скачано") || it.startsWith("Отправлено") ||
                        it.contains("подключён")
                    ) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
            val manifest = lastManifest ?: if (kind == CloudKind.YANDEX) {
                cloud.lastYandexManifest()
            } else {
                google.lastManifest
            }
            if (manifest != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Версия ${manifest.version} · ${manifest.device}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (manifest.attachmentsSize > 0L) {
                        "На Диске: база ${formatBytes(manifest.size)} · файлы " +
                            "${manifest.attachments} · ${formatBytes(manifest.attachmentsSize)}"
                    } else {
                        "На Диске: база ${formatBytes(manifest.size)} · файлов " +
                            "${manifest.attachments} (размер не указан)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val action = confirm
    if (action != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(if (action == CloudAction.SEND) "Отправить на Диск?" else "Скачать с Диска?")
            },
            text = {
                Text(
                    if (action == CloudAction.SEND) {
                        "Текущая база и вложения заменят резервную копию на Диске."
                    } else if (lazyAttachments) {
                        "База будет скачана сразу. Вложения останутся на Диске и будут " +
                            "загружаться по одному при открытии в заметках. Перед заменой " +
                            "будет создана резервная копия."
                    } else {
                        "Данные с Диска заменят текущую базу и вложения. Перед заменой будет создана резервная копия."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        if (action == CloudAction.SEND) send() else receive()
                    },
                ) {
                    Text(if (action == CloudAction.SEND) "Отправить" else "Скачать")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text("Отмена") }
            },
        )
    }
}

private fun formatBytes(value: Long): String {
    if (value <= 0) return "0 Б"
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var size = value.toDouble()
    var index = 0
    while (size >= 1024 && index < units.lastIndex) {
        size /= 1024
        index++
    }
    return if (index == 0) "${size.toInt()} ${units[index]}"
    else String.format(java.util.Locale.US, "%.1f %s", size, units[index])
}
