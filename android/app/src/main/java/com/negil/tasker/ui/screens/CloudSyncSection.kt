package com.negil.tasker.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.negil.tasker.data.CloudManifest
import com.negil.tasker.data.CloudSyncAction
import com.negil.tasker.data.CloudSyncController
import com.negil.tasker.data.SftpConnectionMonitor
import com.negil.tasker.data.SftpSync
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.ui.model.AttachmentStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CloudAction {
    SEND, RECEIVE,
}

@Composable
fun CloudSyncSection(
    repository: TaskerRepository,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val sftp = remember(context, repository) {
        SftpSync(
            context,
            repository,
            context.getSharedPreferences("tasker_cloud", Context.MODE_PRIVATE),
        )
    }
    val scope = rememberCoroutineScope()
    val syncState by CloudSyncController.state.collectAsState()
    val connection by SftpConnectionMonitor.state.collectAsState()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    var sftpHost by remember { mutableStateOf(sftp.host()) }
    var sftpPort by remember { mutableStateOf(sftp.port().toString()) }
    var sftpUser by remember { mutableStateOf(sftp.user()) }
    var sftpPassword by remember { mutableStateOf(sftp.password()) }
    var sftpRoot by remember { mutableStateOf(sftp.root()) }
    var sftpEditing by remember { mutableStateOf(!sftp.isConfigured()) }
    var sftpFingerprint by remember { mutableStateOf(sftp.fingerprint()) }
    var lazyAttachments by remember { mutableStateOf(sftp.lazyAttachments()) }
    var localStats by remember { mutableStateOf(AttachmentStats(0, 0)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<CloudAction?>(null) }
    var confirmNewer by remember { mutableStateOf<Int?>(null) }
    var lastManifest by remember { mutableStateOf<CloudManifest?>(null) }
    var handledCompletionAt by rememberSaveable { mutableStateOf(0L) }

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
                .onSuccess {
                    message = it
                    messageIsError = false
                }
                .onFailure {
                    message = it.message ?: it.javaClass.simpleName
                    messageIsError = true
                }
            busy = false
        }
    }

    fun requestNotificationPermission() {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun send() {
        requestNotificationPermission()
        CloudSyncController.start(
            context = context,
            provider = "sftp",
            action = CloudSyncAction.SEND,
            lazyAttachments = false,
        )
    }

    fun receive() {
        requestNotificationPermission()
        CloudSyncController.start(
            context = context,
            provider = "sftp",
            action = CloudSyncAction.RECEIVE,
            lazyAttachments = lazyAttachments,
        )
    }

    fun requestSend() {
        val remote = connection.version
        val local = sftp.localVersion()
        if (remote != null && local >= 0 && remote > local) {
            confirmNewer = remote
        } else {
            confirm = CloudAction.SEND
        }
    }

    LaunchedEffect(syncState.completedAt) {
        if (syncState.completedAt == 0L ||
            syncState.completedAt == handledCompletionAt
        ) {
            return@LaunchedEffect
        }
        handledCompletionAt = syncState.completedAt
        message = syncState.message
        messageIsError = syncState.error
        syncState.manifest?.let { lastManifest = it }
        if (syncState.action == CloudSyncAction.RECEIVE) {
            refreshLocalStats()
            onDataChanged()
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
                        sftp.setLazyAttachments(it)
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

            val connected = sftp.isConfigured()
            val online = connection.online
            if (connected && !sftpEditing) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        when {
                            online == true -> "Сервер доступен"
                            online == false -> "Нет связи с сервером"
                            connection.checking -> "Проверка связи…"
                            else -> "Сервер настроен"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            online == false -> MaterialTheme.colorScheme.error
                            online == true -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (online == false && !connection.error.isNullOrBlank()) {
                        Text(
                            connection.error.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        "${sftp.user()}@${sftp.host()}:${sftp.port()} · /${sftp.root()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sftpFingerprint.isNotBlank()) {
                        Text(
                            "Fingerprint: $sftpFingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = { sftpEditing = true }) { Text("Изменить") }
                        if (sftpFingerprint.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    sftp.clearFingerprint()
                                    sftpFingerprint = ""
                                    message = "Отпечаток ключа сброшен"
                                },
                            ) { Text("Сбросить ключ") }
                        }
                        TextButton(
                            onClick = {
                                sftp.save("", 22, "", "", "tasker")
                                sftpHost = ""
                                sftpUser = ""
                                sftpPassword = ""
                                sftpRoot = "tasker"
                                sftpEditing = true
                                message = "SFTP отключён"
                            },
                        ) { Text("Отключить") }
                    }
                }
            } else {
                OutlinedTextField(
                    value = sftpHost,
                    onValueChange = { sftpHost = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Хост") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sftpPort,
                        onValueChange = { sftpPort = it.filter { c -> c.isDigit() } },
                        modifier = Modifier.width(120.dp),
                        label = { Text("Порт") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = sftpUser,
                        onValueChange = { sftpUser = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Пользователь") },
                        singleLine = true,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sftpPassword,
                    onValueChange = { sftpPassword = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Пароль") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sftpRoot,
                    onValueChange = { sftpRoot = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Папка на сервере") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val port = sftpPort.toIntOrNull() ?: 22
                            sftp.save(sftpHost, port, sftpUser, sftpPassword, sftpRoot)
                            sftpEditing = false
                            showResult {
                                val result = sftp.test()
                                sftpFingerprint = sftp.fingerprint()
                                result
                            }
                        },
                        enabled = !busy && sftpHost.isNotBlank() && sftpUser.isNotBlank() &&
                            sftpPassword.isNotBlank(),
                    ) {
                        Text(if (connected) "Сохранить" else "Подключить")
                    }
                    if (connected) {
                        TextButton(
                            onClick = {
                                sftpEditing = false
                                sftpHost = sftp.host()
                                sftpUser = sftp.user()
                                sftpPassword = sftp.password()
                                sftpRoot = sftp.root()
                                message = null
                            },
                        ) { Text("Отмена") }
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
                    onClick = { requestSend() },
                    enabled = !busy && !syncState.running && connected && online == true,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Отправить")
                }
                Button(
                    onClick = { confirm = CloudAction.RECEIVE },
                    enabled = !busy && !syncState.running && connected && online == true,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Скачать")
                }
            }

            if (syncState.running) {
                Spacer(Modifier.height(10.dp))
                Text(
                    buildString {
                        append(syncState.stage.ifBlank { "Обмен с сервером" })
                        if (syncState.total > 0) {
                            append(" · ${syncState.done}/${syncState.total}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                if (syncState.progress > 0f) {
                    LinearProgressIndicator(
                        progress = { syncState.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (syncState.bytesTotal > 0L) {
                    val elapsed = (System.currentTimeMillis() - syncState.startedAt) / 1000L
                    val speed = if (elapsed > 0) {
                        syncState.bytesDone / elapsed
                    } else {
                        0L
                    }
                    Text(
                        "${formatBytes(syncState.bytesDone)} из " +
                            "${formatBytes(syncState.bytesTotal)} · " +
                            "${formatBytes(speed)}/с",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (busy) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Подключение…", style = MaterialTheme.typography.bodySmall)
                }
            }
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (messageIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            syncState.pendingWarning?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (syncState.error && syncState.action != null && syncState.provider != null) {
                TextButton(
                    onClick = {
                        CloudSyncController.start(
                            context = context,
                            provider = syncState.provider!!,
                            action = syncState.action!!,
                            lazyAttachments = syncState.action == CloudSyncAction.RECEIVE &&
                                lazyAttachments,
                        )
                    },
                    enabled = !syncState.running,
                ) {
                    Text("Повторить")
                }
            }
            val localVersion = sftp.localVersion()
            val hasUnsentChanges = sftp.hasLocalChanges()
            val manifest = lastManifest ?: sftp.lastManifest
            Spacer(Modifier.height(8.dp))
            Text(
                buildString {
                    if (manifest != null) {
                        append("На сервере: v").append(manifest.version)
                        manifest.device.takeIf { it.isNotBlank() }?.let {
                            append(" · ").append(it)
                        }
                        manifest.updatedAt?.takeIf { it.isNotBlank() }?.let {
                            append(" · ").append(formatServerDate(it))
                        }
                    } else if (connected) {
                        append("Сервер настроен · версии нет")
                    } else {
                        append("Сервер не настроен")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                buildString {
                    append(if (localVersion >= 0) "На телефоне: v$localVersion" else "На телефоне: —")
                    if (hasUnsentChanges) append(" · есть изменения")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when {
                    manifest == null && localVersion < 0 -> "Синхронизация ещё не выполнялась"
                    manifest == null -> "Версия на сервере не найдена"
                    localVersion < 0 -> "Телефон ещё не синхронизировался"
                    hasUnsentChanges -> "Есть неотправленные изменения"
                    localVersion == manifest.version -> "Версии совпадают"
                    localVersion < manifest.version -> "На сервере новее"
                    else -> "На телефоне новее"
                },
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    hasUnsentChanges -> MaterialTheme.colorScheme.tertiary
                    manifest != null && localVersion == manifest.version ->
                        MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (manifest != null) {
                Text(
                    if (manifest.attachmentsSize > 0L) {
                        "База ${formatBytes(manifest.size)} · файлы " +
                            "${manifest.attachments} · ${formatBytes(manifest.attachmentsSize)}"
                    } else {
                        "База ${formatBytes(manifest.size)} · файлов " +
                            "${manifest.attachments} (размер не указан)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val newer = confirmNewer
    if (newer != null) {
        AlertDialog(
            onDismissRequest = { confirmNewer = null },
            title = { Text("На сервере более новая версия") },
            text = {
                Text(
                    "На сервере версия v$newer, локально синхронизирована " +
                        "v${sftp.localVersion()}. Отправка перезапишет серверную версию.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmNewer = null
                        confirm = CloudAction.SEND
                    },
                ) { Text("Всё равно отправить") }
            },
            dismissButton = {
                TextButton(onClick = { confirmNewer = null }) { Text("Отмена") }
            },
        )
    }

    val action = confirm
    if (action != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(if (action == CloudAction.SEND) "Отправить на сервер?" else "Скачать с сервера?")
            },
            text = {
                val remoteVersion = (lastManifest ?: sftp.lastManifest)?.version
                val phoneVersion = sftp.localVersion()
                Text(
                    if (action == CloudAction.SEND) {
                        buildString {
                            append("Текущая база и вложения заменят резервную копию на SFTP-сервере.")
                            if (remoteVersion != null && phoneVersion >= 0 &&
                                remoteVersion != phoneVersion
                            ) {
                                append(
                                    "\n\nНа сервере v$remoteVersion, на телефоне " +
                                        "v$phoneVersion. Отправка перезапишет версию на сервере.",
                                )
                            }
                        }
                    } else if (lazyAttachments) {
                        "База будет скачана сразу. Вложения останутся на сервере и будут " +
                            "загружаться по одному при открытии в заметках. Перед заменой " +
                            "будет создана резервная копия."
                    } else {
                        "Данные с сервера заменят текущую базу и вложения. Перед заменой будет создана резервная копия."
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

private fun formatServerDate(raw: String): String = runCatching {
    java.time.Instant.parse(raw)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern(
            "d MMM, HH:mm",
            java.util.Locale.forLanguageTag("ru"),
        ))
}.getOrElse { raw.take(16).replace('T', ' ') }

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
